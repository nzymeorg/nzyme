import React from 'react'

function ConfigurationValue (props) {
  if (props.value) {
    return <span>{String(props.value)}</span>
  } else {
    if (props.boolean) {
      return <span>false</span>
    } else {
      if (props.required) {
        return (
                    <React.Fragment>
                        <i>(none)</i>{' '}
                        <strong className="text-danger">(required setting)</strong>
                    </React.Fragment>
        )
      } else {
        return <i>(none)</i>
      }
    }
  }
}

export default ConfigurationValue
